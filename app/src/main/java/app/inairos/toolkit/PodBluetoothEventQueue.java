package app.inairos.toolkit;

import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One bounded serial worker. Overflow replaces pending work with a cancellation, never motion. */
final class PodBluetoothEventQueue {
    static final int CAPACITY=32;
    private final ArrayDeque<Runnable> queue=new ArrayDeque<>();
    private final ExecutorService worker;
    private boolean draining,closed;
    PodBluetoothEventQueue(String name) {
        worker=Executors.newSingleThreadExecutor(task->{Thread thread=new Thread(task,name);thread.setDaemon(true);return thread;});
    }
    synchronized boolean offer(Runnable task,Runnable overflow) {
        if(closed)return false;
        boolean accepted=queue.size()<CAPACITY;
        if(!accepted)queue.clear();
        queue.addLast(accepted?task:overflow);
        start();return accepted;
    }
    synchronized void replace(Runnable cancellation) {
        if(closed)return;
        queue.clear();queue.addLast(cancellation);start();
    }
    private void start() {
        if(draining)return;
        draining=true;worker.execute(this::drain);
    }
    private void drain() {
        while(true) {
            Runnable task;
            synchronized(this){task=queue.pollFirst();if(task==null){draining=false;return;}}
            try{task.run();}catch(RuntimeException ignored){/* One failed receiver cannot strand the queue. */}
        }
    }
    synchronized void close(){closed=true;queue.clear();worker.shutdownNow();}
}
