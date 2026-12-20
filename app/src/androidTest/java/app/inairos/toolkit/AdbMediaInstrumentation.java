package app.inairos.toolkit;

import java.io.*;
import java.nio.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.*;

/** Simulated transport only; no connections or keys sent to real devices. */
public final class AdbMediaInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args){super.onCreate(args);start();}
    private static byte[] frame(int c,int a,int b,byte[] data){return AdbMediaWire.encode(c,a,b,data);}
    public void onStart(){run(this);}
    static void run(android.app.Instrumentation test){android.os.Bundle out=new android.os.Bundle();String alias=null;String record=null;
        try{
            AdbMediaDevices.init(test.getTargetContext());
            // A receiver that skips debugging authorization must never receive a command.
            ByteArrayOutputStream openReceiver=new ByteArrayOutputStream();
            try(AdbMediaWire legacy=new AdbMediaWire(new ByteArrayInputStream(frame(AdbMediaWire.CNXN,0x01000000,4096,new byte[0])),openReceiver)){
                try{legacy.authorize("unused-test-alias",false);throw new AssertionError("Accepted receiver without debugging authorization");}
                catch(IOException expected){}
            }
            DataInputStream sentToOpen=new DataInputStream(new ByteArrayInputStream(openReceiver.toByteArray()));
            if(AdbMediaWire.read(sentToOpen).command!=AdbMediaWire.CNXN||sentToOpen.available()!=0)
                throw new AssertionError("Sent credentials to an open receiver");
            for(String host:new String[]{"127.0.0.1","8.8.8.8","example.org","cafe","dead","10.1","010.0.0.1","192.168.001.001","fe80::1%3","::ffff:7f00:1","192.168.1.2;echo hi","224.0.0.1"}){
                boolean rejected=false;try{AdbMediaWire.address(host,5555);}catch(IOException expected){rejected=true;}
                if(!rejected)throw new AssertionError("Unsafe/non-local host accepted");
            }
            AdbMediaWire.address("192.168.1.2",5555);
            byte[] valid=frame(AdbMediaWire.CNXN,0x01000000,4096,new byte[]{1,2,3});
            for(int index:new int[]{12,20,24}){byte[] bad=valid.clone();bad[index]^=127;
                boolean rejected=false;try{AdbMediaWire.read(new DataInputStream(new ByteArrayInputStream(bad)));}catch(IOException expected){rejected=true;}
                if(!rejected)throw new AssertionError("Corrupt ADB frame accepted");
            }
            if(!AdbMediaNetwork.matches(3,100,3,100)||AdbMediaNetwork.matches(3,100,3,101)
                    ||AdbMediaNetwork.matches(3,100,4,100)||AdbMediaNetwork.matches(-1,0,3,100)
                    ||AdbMediaNetwork.matches(-1,100,-1,100)||AdbMediaNetwork.matches(3,0,3,0))
                throw new AssertionError("Legacy ADB network consent scope");
            alias=TvRemoteWire.newIdentity("toolkit-adb-test-");
            KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
            if(store.getKey(alias,null).getEncoded()!=null)throw new AssertionError("Private key is exportable");
            RSAPublicKey publicKey=(RSAPublicKey)store.getCertificate(alias).getPublicKey();
            byte[] encoded=AdbMediaWire.publicBytes(publicKey);
            ByteBuffer b=ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN);
            if(encoded.length!=524||b.getInt()!=64||b.getInt(520)!=65537)throw new AssertionError("ADB public key layout");
            byte[] sentKey=android.util.Base64.decode(new String(AdbMediaWire.publicMessage(alias),java.nio.charset.StandardCharsets.UTF_8).split("\\s+")[0],0);
            String shown=new java.math.BigInteger(1,MessageDigest.getInstance("MD5").digest(sentKey)).toString(16).toUpperCase(Locale.ROOT);
            String fingerprint=AdbMediaWire.fingerprint(alias);
            if(!fingerprint.matches("([0-9A-F]{2}:){15}[0-9A-F]{2}")||!fingerprint.replace(":","").endsWith(shown))throw new AssertionError("Fingerprint of the sent key");
            byte[] token=new byte[20];new SecureRandom().nextBytes(token);
            byte[] signature=AdbMediaWire.sign(alias,token);
            Signature verifier=Signature.getInstance("NONEwithRSA");verifier.initVerify(publicKey);
            verifier.update(new byte[]{0x30,0x21,0x30,0x09,0x06,0x05,0x2b,0x0e,0x03,0x02,0x1a,0x05,0,0x04,0x14});verifier.update(token);
            if(!verifier.verify(signature))throw new AssertionError("ADB challenge signature");
            ByteArrayOutputStream script=new ByteArrayOutputStream();
            script.write(frame(AdbMediaWire.AUTH,1,0,token));script.write(frame(AdbMediaWire.AUTH,1,0,token));
            script.write(frame(AdbMediaWire.CNXN,0x01000000,4096,"device::test\0".getBytes()));
            script.write(frame(AdbMediaWire.OKAY,9,1,new byte[0]));
            script.write(frame(AdbMediaWire.WRTE,9,1,"__TOOLKIT_EXIT__0\n".getBytes()));script.write(frame(AdbMediaWire.CLSE,9,1,new byte[0]));
            ByteArrayOutputStream sent=new ByteArrayOutputStream();
            try(AdbMediaWire wire=new AdbMediaWire(new ByteArrayInputStream(script.toByteArray()),sent)){
                wire.authorize(alias,true);wire.media(1);
            }
            DataInputStream packets=new DataInputStream(new ByteArrayInputStream(sent.toByteArray()));
            if(AdbMediaWire.read(packets).command!=AdbMediaWire.CNXN)throw new AssertionError("Missing client handshake");
            if(AdbMediaWire.read(packets).a!=2||AdbMediaWire.read(packets).a!=3)throw new AssertionError("Authorization order");
            AdbMediaWire.Packet command=AdbMediaWire.read(packets);
            if(command.command!=AdbMediaWire.OPEN||!new String(command.data,java.nio.charset.StandardCharsets.UTF_8)
                    .equals("shell:input keyevent 85; echo __TOOLKIT_EXIT__$?\0"))throw new AssertionError("Unexpected shell command");
            for(int action:new int[]{-1,0,7,82,1000})if(AdbMediaWire.mediaKey(action)!=0)throw new AssertionError("Non-media key allowed");
            ByteArrayOutputStream noPrompt=new ByteArrayOutputStream();boolean rejected=false;
            try(AdbMediaWire wire=new AdbMediaWire(new ByteArrayInputStream(script.toByteArray()),noPrompt)){wire.authorize(alias,false);}
            catch(IOException expected){rejected=true;}
            if(!rejected)throw new AssertionError("Runtime opened authorization prompt");
            ByteArrayOutputStream tls=new ByteArrayOutputStream();
            try(AdbMediaWire wire=new AdbMediaWire(new ByteArrayInputStream(frame(AdbMediaWire.STLS,0,0,new byte[0])),tls)){
                wire.authorize(alias,true);throw new AssertionError("TLS silently downgraded");
            }catch(IOException expected){}
            int count=AdbMediaDevices.devices().size();record="test-"+UUID.randomUUID();
            AdbMediaDevices.Device device=new AdbMediaDevices.Device(record,"Test ADB","192.168.1.2",5555,alias);
            AdbMediaDevices.save(device);
            if(AdbMediaDevices.devices().size()!=count+1||!AdbMediaDevices.keys().contains(device.key()))throw new AssertionError("ADB save");
            if(AdbMediaDevices.control(device.key(),1))throw new AssertionError("Hidden/unselected ADB accepted control");
            if(MediaSeek.supported(AdbMediaDevices.state(device.key())))throw new AssertionError("ADB invented timeline");
            if(!AdbMediaDevices.status(device.key()).contains("Trust this network"))
                throw new AssertionError("Migrated receiver must request trust");
            AdbMediaNetwork approved=AdbMediaNetwork.current(test.getTargetContext());
            AdbMediaDevices.trust(device,approved);
            AdbMediaDevices.Device confirmed=AdbMediaDevices.device(device.key());
            if(!approved.permits(confirmed) || !confirmed.alias.equals(alias))
                throw new AssertionError("Explicit trust must preserve the existing receiver key");
            AdbMediaDevices.Device newRoute=new AdbMediaDevices.Device(confirmed.id,confirmed.name,confirmed.host,confirmed.port,confirmed.alias,
                    confirmed.approvedBoot,confirmed.approvedNetwork,"changed-route");
            if(approved.permits(newRoute))throw new AssertionError("Changed route retained consent");
            if(!AdbMediaDevices.ownedLegacyAlias("toolkit-adb-"+java.util.UUID.randomUUID())
                    || AdbMediaDevices.ownedLegacyAlias("toolkit-tv-"+java.util.UUID.randomUUID())
                    || AdbMediaDevices.ownedLegacyAlias("toolkit-adb-test-other"))throw new AssertionError("ADB reset key namespace");
            try{AdbMediaDevices.resetDamaged();throw new AssertionError("Reset allowed for healthy registry");}catch(IOException expected){}
            KeyStore fixtureKeys=KeyStore.getInstance("PKCS12");fixtureKeys.load(null,null);
            String legacy="toolkit-adb-"+UUID.randomUUID(), other="toolkit-tv-"+UUID.randomUUID();
            fixtureKeys.setCertificateEntry(legacy,store.getCertificate(alias));
            fixtureKeys.setCertificateEntry(other,store.getCertificate(alias));
            String fixtureName="synthetic-adb-repair-"+UUID.randomUUID();
            android.content.SharedPreferences fixturePrefs=test.getTargetContext().getSharedPreferences(fixtureName,0);
            try{
                if(!fixturePrefs.edit().putString("devices","damaged fixture").putBoolean("unrelated",true).commit())
                    throw new AssertionError("Recovery fixture storage");
                AdbMediaDevices.clearDamagedStorage(fixturePrefs,fixtureKeys);
                if(fixtureKeys.containsAlias(legacy) || !fixtureKeys.containsAlias(other) || fixturePrefs.contains("devices")
                        || !fixturePrefs.getBoolean("unrelated",false))throw new AssertionError("Scoped damaged ADB list recovery");
            }finally{test.getTargetContext().deleteSharedPreferences(fixtureName);}
            String one="{\"id\":\"synthetic\",\"name\":\"receiver\",\"host\":\"192.168.1.2\",\"port\":5555,\"alias\":\"toolkit-adb-fixture\"}";
            Map<String,AdbMediaDevices.Device> parsed=new HashMap<>();
            if(AdbMediaDevices.readRecords("[null,"+one+"]",parsed) || !parsed.containsKey("adb:synthetic"))
                throw new AssertionError("Malformed registry lost valid peers or allowed destructive rewrite");
            parsed.clear();
            if(AdbMediaDevices.readRecords("["+one+","+one+"]",parsed) || parsed.size()!=1)
                throw new AssertionError("Duplicate registry was writable");
            parsed.clear();
            if(AdbMediaDevices.readRecords("["+"null,".repeat(16)+one+"]",parsed))
                throw new AssertionError("Oversized registry was writable");
            AdbMediaDevices.Device renamed=confirmed.renamed("Renamed test device");
            AdbMediaDevices.save(renamed);
            if(!approved.permits(renamed))
                throw new AssertionError("Rename lost consent");
            try{AdbMediaDevices.trust(confirmed,approved);throw new AssertionError("Stale dialog changed saved device");}
            catch(IOException expected){}
            AdbMediaDevices.forget(device.key());record=null;
            try{AdbMediaDevices.trust(renamed,approved);throw new AssertionError("Stale dialog restored forgotten device");}
            catch(IOException expected){}
            if(AdbMediaDevices.devices().size()!=count)throw new AssertionError("ADB forget changed other records");
            out.putString("result","PASS: legacy LAN and reboot consent, migrated entry, rename/forget/stale confirmation, ADB challenge, fixed media commands and no TLS downgrade");test.finish(-1,out);
        }catch(Throwable e){out.putString("result","FAIL: "+e);test.finish(0,out);}
        finally{if(record!=null)try{AdbMediaDevices.forget("adb:"+record);}catch(Exception ignored){}
            if(alias!=null)TvRemoteWire.deleteIdentity(alias);}
    }
}
