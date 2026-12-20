package app.inairos.toolkit;

import android.app.*;
import android.widget.*;
import java.util.List;

final class WebOsSetupDialog {
    private final Activity owner;
    private final Runnable finished;
    private final WebOsPairing flow;
    private final AlertDialog dialog;
    private final PairingDialog form;
    private boolean enteringAddress;
    private List<WebOsPairing.Row> drawn=List.of();
    private long drawnUntil;
    static WebOsSetupDialog show(Activity activity,Runnable callback){
        return show(activity,callback,null);
    }
    static WebOsSetupDialog show(Activity activity,Runnable callback,String target){
        WebOsSetupDialog setup=new WebOsSetupDialog(activity,callback);setup.open(target);return setup;
    }
    void dismiss(){dialog.dismiss();}
    private WebOsSetupDialog(Activity activity,Runnable callback){
        owner=activity;finished=callback;flow=new WebOsPairing(activity,this::render);
        form=new PairingDialog(activity,"Pair LG TV");dialog=form.dialog;
    }
    private void open(String target){
        dialog.setOnDismissListener(d->{flow.close();finished.run();});
        dialog.show();
        if(target==null||target.isEmpty())flow.start();
        else try{WebOsEndpoint endpoint=WebOsEndpoint.parse(target);flow.manual(endpoint.address().getHostAddress(),Integer.toString(endpoint.port()));}
        catch(java.io.IOException invalid){flow.start();}
        render();
    }
    private void render(){
        if(enteringAddress||!dialog.isShowing()||owner.isFinishing()||drawn.equals(flow.rows()) && drawnUntil==flow.searchUntil())return;
        drawn=flow.rows();drawnUntil=flow.searchUntil();
        boolean waiting=drawn.get(0).id().endsWith(":info");
        long until=drawnUntil;
        if(until!=0)form.searching(until);
        else form.step(waiting?drawn.get(0).title():"Choose an option.");
        if(waiting)form.note(until!=0?"Keep your LG TV awake.":text(drawn.get(0)));
        for(WebOsPairing.Row row:drawn){
            if(row.id().endsWith(":info")){
                if(row!=drawn.get(0))form.note(row.title()+"\n"+text(row));
            }else form.choice(row.title(),text(row),()->{
                if(row.id().endsWith(":done")&&!flow.paired.isEmpty())dialog.dismiss();else flow.choose(row.id());
            });
        }
        boolean searching=until!=0 || drawn.stream().anyMatch(row->row.id().contains(":host/")
                ||row.id().endsWith(":retry"));
        if(searching)form.link("Enter IP address",this::addressForm);
    }
    private static String text(WebOsPairing.Row row){return row.hint().isEmpty()?row.detail():row.detail()+"\n"+row.hint();}
    private void addressForm(){
        enteringAddress=true;
        form.step("Find the IP address in the TV’s network settings.");
        EditText ip=form.field("Local IP address","",15,PairingDialog.ADDRESS);
        EditText port=form.field("Secure port",String.format(java.util.Locale.ROOT,"%d",WebOsEndpoint.DEFAULT_PORT),5,PairingDialog.DIGITS);
        form.main("Pair",()->{
            String addr=ip.getText().toString().trim(),number=port.getText().toString().trim();
            try{WebOsDiscovery.address(addr);}catch(java.io.IOException invalid){ip.setError("Enter the TV’s local IPv4 address");return;}
            try{WebOsEndpoint.port(number,65535);}catch(java.io.IOException invalid){port.setError(invalid.getMessage());return;}
            try{flow.manual(addr,number);back();}
            catch(java.io.IOException invalid){ip.setError(invalid.getMessage());}
        });
        form.link("Back to search",this::back);
        ip.requestFocus();
    }
    private void back(){enteringAddress=false;drawn=List.of();render();}
}
