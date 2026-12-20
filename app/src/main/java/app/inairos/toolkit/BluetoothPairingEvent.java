package app.inairos.toolkit;

import java.util.Locale;

/** Bounded, immutable pairing status. Peer identity and keys are never persisted or logged. */
final class BluetoothPairingEvent {
    static final int READY=1, UNAVAILABLE=2, CHALLENGE=3, SUBMITTED=4, CLEARED=5;
    static final int NONE=0, CAPABILITY=1, PERMISSION=2, UNINITIALIZED=3, ATTRIBUTION=4,
            TRUST=5, UNSUPPORTED=6, MALFORMED=7, EXPIRED=8, OWNER_LOST=9,
            PEER_MISMATCH=10, RADIO_OFF=11, BOND_FINISHED=12, SUBMISSION_REJECTED=13,
            SUBMISSION_UNKNOWN=14, CANCELLED=15, BUSY=16,
            // A fresh pairing request arrived but Android did not mark the device as bonding.
            NOT_BONDING=17;
    static final int COMPARISON=2, CONSENT=3;
    static final long MAX_SESSION_MS=120_000L;
    static final int MAX_LABEL=80;

    final long operation, observationId, challenge, deadlineElapsed;
    final int event, reason, variant, key;
    final String address, label;

    private BluetoothPairingEvent(long operation,long observationId,long challenge,int event,int reason,
            int variant,int key,String address,String label,long deadlineElapsed) {
        this.operation=operation;this.observationId=observationId;this.challenge=challenge;this.event=event;this.reason=reason;
        this.variant=variant;this.key=key;this.address=address;this.label=label;
        this.deadlineElapsed=deadlineElapsed;
    }

    static BluetoothPairingEvent copy(long operation,long challenge,int event,int reason,
            int variant,int key,String address,String label,long deadlineElapsed) {
        if(operation<=0||deadlineElapsed<=0||event<READY||event>CLEARED||reason<NONE||reason>NOT_BONDING
                ||challenge<0||address==null||label==null||label.length()>MAX_LABEL)return null;
        boolean prompt=event==CHALLENGE||event==SUBMITTED;
        if(prompt) {
            if(challenge==0||!validAddress(address)||!supported(variant,key))return null;
        } else if(challenge!=0||variant!=-1||key!=-1||!address.isEmpty()||!label.isEmpty())return null;
        if(!label.equals(cleanLabel(label)))return null;
        return new BluetoothPairingEvent(operation,0,challenge,event,reason,variant,key,address,label,deadlineElapsed);
    }

    static BluetoothPairingEvent copyObserved(long operation,long observationId,long challenge,
            int event,int reason,int variant,int key,String address,String label,long deadlineElapsed) {
        if(observationId<=0||event!=CHALLENGE&&event!=SUBMITTED)return null;
        return withObservation(copy(operation,challenge,event,reason,variant,key,address,label,deadlineElapsed),observationId);
    }
    static BluetoothPairingEvent withObservation(BluetoothPairingEvent event,long observationId) {
        if(event==null||observationId<=0||event.event!=CHALLENGE&&event.event!=SUBMITTED)return null;
        return new BluetoothPairingEvent(event.operation,observationId,event.challenge,event.event,event.reason,
                event.variant,event.key,event.address,event.label,event.deadlineElapsed);
    }

    static boolean supported(int variant,int key) {
        return variant==COMPARISON&&key>=0&&key<=999999||variant==CONSENT&&key==-1;
    }
    static boolean validAddress(String value) {
        if(value==null||value.length()!=17)return false;
        for(int i=0;i<17;i++) {
            char c=value.charAt(i);
            if(i%3==2) { if(c!=':')return false; }
            else if(!(c>='0'&&c<='9'||c>='A'&&c<='F'))return false;
        }
        return true;
    }
    static String cleanLabel(String value) {
        if(value==null)return "";
        StringBuilder result=new StringBuilder();
        for(int i=0;i<value.length()&&result.length()<MAX_LABEL;i++) {
            char c=value.charAt(i);
            if(Character.isISOControl(c)||Character.getType(c)==Character.FORMAT
                    ||Character.isSurrogate(c))continue;
            result.append(c);
        }
        return result.toString().trim();
    }
    boolean isChallenge(){return event==CHALLENGE;}
    String code(){return variant==COMPARISON?String.format(Locale.US,"%06d",key):"";}
}
