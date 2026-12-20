package app.inairos.toolkit;

/** Explicit Pod actions: at most one STOP and one START, never replays uncertain work. */
final class PodShizukuPolicy {
    static final int START=1,STOP=2,RESTART=3;
    enum Step{WAIT,SEND_START,SEND_STOP,CONFIRMED,UNKNOWN,MISSING_KEY}
    private final int operation;private final long began;private boolean stopSent,startSent,sawRunning,complete;
    PodShizukuPolicy(int operation,long now,boolean running){
        if(operation<START||operation>RESTART||now<0)throw new IllegalArgumentException();
        this.operation=operation;began=now;sawRunning=running;
    }
    Step next(long now,boolean running,boolean key){
        if(complete)return Step.WAIT;
        if(running)sawRunning=true;
        if(operation==START&&running||operation==STOP&&stopSent&&sawRunning&&!running||operation==RESTART&&startSent&&running){complete=true;return Step.CONFIRMED;}
        if(now<began||now-began>=ShizukuOpenRetrySession.TIMEOUT_MS){complete=true;return Step.UNKNOWN;}
        if(!key){complete=true;return Step.MISSING_KEY;}
        if(operation==START){if(!startSent){startSent=true;return Step.SEND_START;}}
        else if(!stopSent){stopSent=true;return Step.SEND_STOP;}
        else if(operation==RESTART&&sawRunning&&!running&&!startSent){startSent=true;return Step.SEND_START;}
        return Step.WAIT;
    }
}
