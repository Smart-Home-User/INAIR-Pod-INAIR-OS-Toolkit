package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.List;

/** One visible search-and-save flow for a TV, shared by the round widget and the foreground settings dialog. */
interface TvSetup extends AutoCloseable {
    void search();
    /** Continue with an address the owner entered or that a paused search returned. */
    void pair(String address);
    void searchAgain();
    String searchAgainLabel();
    /** The address to retry once Android lets Toolkit use the network ("" to search again), or null. */
    String blockedTarget();
    @Override void close();

    /** Devices set up through a search, an address and one confirmation or code. */
    enum Brand {
        SAMSUNG("Samsung TV","Samsung TV",SamsungTv.PREFIX), ROKU("Roku","Roku",RokuTv.PREFIX),
        FIRE_TV("Amazon Fire TV","Fire TV",FireTv.PREFIX), APPLE_TV("Apple TV","Apple TV",AppleTv.PREFIX),
        VIZIO("Vizio TV","Vizio TV",VizioTv.PREFIX);
        final String title,brief;
        private final String prefix;
        Brand(String title,String brief,String prefix){this.title=title;this.brief=brief;this.prefix=prefix;}
        boolean streaming(){return this!=SAMSUNG && this!=VIZIO;}
        /** Nobody has tried these with a real device yet. */
        boolean untested(){return this==ROKU || this==APPLE_TV || this==VIZIO;}
        /** The brand of a device saved here, or null. */
        static Brand of(String id){
            for(Brand brand:values())if(id.startsWith(brand.prefix))return brand;
            return null;
        }
        static boolean saved(Context c,String id){Brand brand=of(id);return brand!=null && brand.records(c).contains(id);}
        SharedPreferences records(Context c){
            return switch(this){
                case SAMSUNG -> SamsungTv.records(c);case ROKU -> RokuTv.records(c);
                case FIRE_TV -> FireTv.records(c);case APPLE_TV -> AppleTv.records(c);case VIZIO -> VizioTv.records(c);
            };
        }
        List<String> keys(Context c){
            return switch(this){
                case SAMSUNG -> SamsungTv.keys(c);case ROKU -> RokuTv.keys(c);
                case FIRE_TV -> FireTv.keys(c);case APPLE_TV -> AppleTv.keys(c);case VIZIO -> VizioTv.keys(c);
            };
        }
        String label(Context c,String id){
            return switch(this){
                case SAMSUNG -> SamsungTv.label(c,id);case ROKU -> RokuTv.label(c,id);
                case FIRE_TV -> FireTv.label(c,id);case APPLE_TV -> AppleTv.label(c,id);case VIZIO -> VizioTv.label(c,id);
            };
        }
        /** The address shown under the name in Paired devices. */
        String address(Context c,String id){
            return switch(this){
                case SAMSUNG -> SamsungTv.address(c,id);case ROKU -> RokuTv.address(c,id);
                case FIRE_TV -> FireTv.host(c,id);case APPLE_TV -> AppleTv.host(c,id);case VIZIO -> VizioTv.host(c,id);
            };
        }
        boolean forget(Context c,String id){
            boolean forgotten=switch(this){
                case SAMSUNG -> SamsungTv.forget(c,id);case ROKU -> RokuTv.forget(c,id);
                case FIRE_TV -> FireTv.forget(c,id);case APPLE_TV -> AppleTv.forget(c,id);case VIZIO -> VizioTv.forget(c,id);
            };
            if(forgotten)VoiceTv.forget(c,id);
            return forgotten;
        }
        TvSetup setup(Context c,java.util.concurrent.Executor work,SamsungTvSetup.View view){
            return switch(this){
                case SAMSUNG -> new SamsungTvSetup(c,work,view);
                case ROKU -> new RokuSetup(c,work,view);
                case FIRE_TV -> new FireTvSetup(c,work,view);
                case APPLE_TV -> new AppleTvSetup(c,work,view);
                case VIZIO -> new VizioSetup(c,work,view);
            };
        }
    }
}
