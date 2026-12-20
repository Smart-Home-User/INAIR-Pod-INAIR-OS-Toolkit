package app.inairos.toolkit;

import java.util.function.LongSupplier;

/** One helper-owned session; all access is serialized by the helper's authority gate. */
final class BluetoothPairingPolicy {
    final long operation;
    private final LongSupplier tokens;
    private long deadline, radioEpoch, challenge;
    private String peer, requestPeer, label="";
    private int variant=-1,key=-1;
    private boolean active=true,ready,consumed;

    BluetoothPairingPolicy(long operation,long deadline,long now,LongSupplier tokens) {
        if(operation<=0||!validDeadline(deadline,now)||tokens==null)throw new IllegalArgumentException();
        this.operation=operation;this.deadline=deadline;this.tokens=tokens;
    }
    static boolean validDeadline(long deadline,long now) {
        return now>=0&&deadline>now&&deadline-now<=BluetoothPairingEvent.MAX_SESSION_MS;
    }
    boolean active(){return active;}
    long deadline(){return deadline;}
    String peer(){return peer;}
    String requestPeer(){return requestPeer;}
    long radioEpoch(){return radioEpoch;}

    BluetoothPairingEvent ready(long now) {
        if(!current(now))return expire(now);
        ready=true;return status(BluetoothPairingEvent.READY,BluetoothPairingEvent.NONE);
    }
    BluetoothPairingEvent bind(long epoch,String address,long shortened,long now) {
        if(!current(now))return expire(now);
        if(epoch<=0||!validDeadline(shortened,now)
                ||address!=null&&!BluetoothPairingEvent.validAddress(address))
            return end(BluetoothPairingEvent.MALFORMED);
        if(radioEpoch!=0&&radioEpoch!=epoch||peer!=null&&address!=null&&!peer.equals(address))
            return end(BluetoothPairingEvent.PEER_MISMATCH);
        radioEpoch=epoch;deadline=Math.min(deadline,shortened);
        if(address!=null)peer=address;
        if(requestPeer!=null&&peer!=null&&!peer.equals(requestPeer)) {
            clearRequest();return status(BluetoothPairingEvent.CLEARED,BluetoothPairingEvent.PEER_MISMATCH);
        }
        return publish();
    }
    BluetoothPairingEvent observe(String address,String name,int type,int value,long now) {
        if(!current(now))return expire(now);
        if(otherPeer(address))return null;
        // A new genuine request invalidates every previous button/token, even for the same peer.
        clearRequest();
        if(!BluetoothPairingEvent.validAddress(address))return status(BluetoothPairingEvent.UNAVAILABLE,BluetoothPairingEvent.MALFORMED);
        if(type!=BluetoothPairingEvent.COMPARISON&&type!=BluetoothPairingEvent.CONSENT)
            return status(BluetoothPairingEvent.UNAVAILABLE,BluetoothPairingEvent.UNSUPPORTED);
        if(type==BluetoothPairingEvent.CONSENT)value=-1;
        if(!BluetoothPairingEvent.supported(type,value))return status(BluetoothPairingEvent.UNAVAILABLE,BluetoothPairingEvent.MALFORMED);
        if(peer!=null&&!peer.equals(address))return status(BluetoothPairingEvent.CLEARED,BluetoothPairingEvent.PEER_MISMATCH);
        requestPeer=address;label=BluetoothPairingEvent.cleanLabel(name);variant=type;key=value;
        return publish();
    }
    private BluetoothPairingEvent publish() {
        if(!ready||consumed||requestPeer==null||peer==null||radioEpoch==0||!peer.equals(requestPeer))return null;
        if(challenge==0) {
            challenge=tokens.getAsLong();
            if(challenge<=0)return end(BluetoothPairingEvent.CAPABILITY);
        }
        return prompt(BluetoothPairingEvent.CHALLENGE,BluetoothPairingEvent.NONE);
    }
    /** Consumes before the platform call; no retry can acquire this token again. */
    BluetoothPairingEvent consume(long token,long now) {
        if(!canRespond(token,now))return null;
        consumed=true;return prompt(BluetoothPairingEvent.SUBMITTED,BluetoothPairingEvent.NONE);
    }
    boolean canRespond(long token,long now) {
        return current(now)&&ready&&!consumed&&challenge!=0&&token==challenge
                &&peer!=null&&peer.equals(requestPeer)&&radioEpoch!=0;
    }
    boolean consumed(long token){return active&&consumed&&challenge==token;}
    BluetoothPairingEvent submissionFailure(int reason) {return end(reason);}
    BluetoothPairingEvent unavailable(int reason) {
        if(!active)return null;
        active=false;clearRequest();return status(BluetoothPairingEvent.UNAVAILABLE,reason);
    }
    BluetoothPairingEvent expire(long now) {
        return active&&now>=deadline?end(BluetoothPairingEvent.EXPIRED):null;
    }
    BluetoothPairingEvent end(int reason) {
        if(!active)return null;
        active=false;clearRequest();return status(BluetoothPairingEvent.CLEARED,reason);
    }
    boolean current(long now){return active&&now>=0&&now<deadline;}
    boolean otherPeer(String address){return peer!=null&&BluetoothPairingEvent.validAddress(address)&&!peer.equals(address);}
    private void clearRequest(){challenge=0;requestPeer=null;label="";variant=-1;key=-1;consumed=false;}
    private BluetoothPairingEvent status(int event,int reason) {
        return BluetoothPairingEvent.copy(operation,0,event,reason,-1,-1,"","",deadline);
    }
    private BluetoothPairingEvent prompt(int event,int reason) {
        return BluetoothPairingEvent.copy(operation,challenge,event,reason,variant,key,peer,label,deadline);
    }
}
