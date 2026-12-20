package app.inairos.toolkit;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

/** Ephemeral native metadata received by the managed APK. Confirmation stays in the helper. */
final class BluetoothPairingAppObserver implements AutoCloseable {
    interface Listener {
        void request(String address,String label,int variant,int key);
        void ended(String address,int reason);
    }
    private static final String PAIRING_CANCEL="android.bluetooth.device.action.PAIRING_CANCEL";
    private final Context context;
    private final Listener listener;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context ignored,Intent intent){receive(intent);}
    };
    private boolean active,closed,registered;
    private int diagnostics=32;

    BluetoothPairingAppObserver(Context context,Listener listener){
        this.context=context==null?null:context.getApplicationContext();this.listener=listener;
    }
    boolean start(){
        if(closed||active||context==null||listener==null)return false;
        try {
            ApplicationInfo info=context.getApplicationInfo();
            ApplicationInfo installed=context.getPackageManager().getApplicationInfo(BuildConfig.APPLICATION_ID,0);
            if(Build.VERSION.SDK_INT!=34||info==null||installed==null
                    ||Process.myUid()!=info.uid||Process.myUid()!=installed.uid
                    ||!BuildConfig.APPLICATION_ID.equals(context.getPackageName())
                    ||!BuildConfig.APPLICATION_ID.equals(info.packageName)
                    ||!BuildConfig.APPLICATION_ID.equals(installed.packageName)
                    ||context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){
                close();trace("capability",false);return false;
            }
            IntentFilter filter=new IntentFilter(BluetoothDevice.ACTION_PAIRING_REQUEST);
            filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);filter.addAction(PAIRING_CANCEL);
            filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);filter.addAction(Intent.ACTION_SCREEN_OFF);
            // Set active before registration to contain synchronous fixture/reentrant delivery.
            active=true;
            context.registerReceiver(receiver,filter,null,main,Context.RECEIVER_EXPORTED);
            registered=true;
            if(closed){unregister();return false;}
            trace("registered",true);return true;
        } catch(PackageManager.NameNotFoundException|RuntimeException failure){
            // A registration implementation may attach before throwing.
            active=false;closed=true;try{context.unregisterReceiver(receiver);}catch(RuntimeException ignored){}
            registered=false;trace("registration",false);return false;
        }
    }
    boolean active(){return active&&!closed;}
    private void receive(Intent intent){
        if(Build.VERSION.SDK_INT!=34||!active())return;
        try {
            if(intent==null){end(null,BluetoothPairingEvent.MALFORMED);return;}
            String action=intent.getAction();
            if(Intent.ACTION_SCREEN_OFF.equals(action)){end(null,BluetoothPairingEvent.OWNER_LOST);return;}
            if(BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)){
                if(intent.getIntExtra(BluetoothAdapter.EXTRA_STATE,BluetoothAdapter.ERROR)!=BluetoothAdapter.STATE_ON)
                    end(null,BluetoothPairingEvent.RADIO_OFF);
                return;
            }
            if(!BluetoothDevice.ACTION_PAIRING_REQUEST.equals(action)
                    &&!BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)&&!PAIRING_CANCEL.equals(action))return;
            BluetoothDevice device=intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE,BluetoothDevice.class);
            String address=device==null?null:device.getAddress();
            if(!BluetoothPairingEvent.validAddress(address)){end(null,BluetoothPairingEvent.MALFORMED);return;}
            if(PAIRING_CANCEL.equals(action)){end(address,BluetoothPairingEvent.CANCELLED);return;}
            if(BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)){
                if(intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE,BluetoothDevice.ERROR)!=BluetoothDevice.BOND_BONDING)
                    end(address,BluetoothPairingEvent.BOND_FINISHED);
                return;
            }
            int variant=intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT,-1);
            int key=variant==BluetoothPairingEvent.CONSENT?-1:intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY,-1);
            if(!BluetoothPairingEvent.supported(variant,key)){end(address,BluetoothPairingEvent.UNSUPPORTED);return;}
            String label=BluetoothPairingEvent.cleanLabel(intent.getStringExtra(BluetoothDevice.EXTRA_NAME));
            trace("request",true);if(active())listener.request(address,label,variant,key);
        } catch(RuntimeException malformed){end(null,BluetoothPairingEvent.MALFORMED);}
    }
    private void end(String address,int reason){
        trace("ended",address!=null);
        if(active())try{listener.ended(address,reason);}catch(RuntimeException ignored){}
    }
    private void trace(String category,boolean present){
        if(!BuildConfig.DIAGNOSTICS||diagnostics<=0)return;
        diagnostics--;
        try{Log.i("INAIRBtPairing","app observer="+category+" present="+present);}catch(RuntimeException ignored){}
    }
    private void unregister(){
        if(registered){registered=false;try{context.unregisterReceiver(receiver);}catch(RuntimeException ignored){}}
    }
    @Override public void close(){if(closed)return;closed=true;active=false;unregister();}
}
