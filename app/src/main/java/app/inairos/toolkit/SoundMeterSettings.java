package app.inairos.toolkit;
import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;
/** Shared calibration entry; keeps the existing verified-input scope and explicit Save. */
final class SoundMeterSettings {
    private SoundMeterSettings() {}
    static final String NO_READING = "Open Sound Meter and wait for a live reading first. Calibration is saved for "
            + "that microphone only. Readings stay estimates until you calibrate against a real meter.";

    static AlertDialog show(Activity host, Runnable changed) {
        final String profile = AppPreferences.getSoundMeterCalibrationProfile(host);
        if (profile == null || profile.isEmpty()) {
            return ToolkitDialog.builder(host)
                    .setTitle("Sound Meter calibration")
                    .setMessage(NO_READING)
                    .setPositiveButton("OK", null).show();

        }
        final String profileLabel = AppPreferences.getSoundMeterCalibrationProfileLabel(host);
        return SoundCalibrationDialog.show(host, profileLabel,
                Math.round(AppPreferences.getSoundMeterCalibrationOffset(host, profile)),
                value -> {
                    AppPreferences.setSoundMeterCalibrationOffset(host, profile, value);
                    Toast.makeText(host, "Saved for this input only",
                            Toast.LENGTH_SHORT).show();
                    changed.run();
                });
    }

    static AlertDialog showForLiveInput(Activity host,String verifiedProfile,java.util.function.BooleanSupplier stillVerified,Runnable changed) {
        return SoundCalibrationDialog.show(host,"Current verified microphone input",
                Math.round(AppPreferences.getSoundMeterCalibrationOffset(host,verifiedProfile)),value->{
                    if(!saveVerifiedOffset(host,verifiedProfile,value,stillVerified)){
                        Toast.makeText(host,"Live input is no longer verified. Start a new reading before calibrating.",Toast.LENGTH_LONG).show();return;
                    }
                    Toast.makeText(host,"Saved for this input only",Toast.LENGTH_SHORT).show();changed.run();
                });
    }
    static boolean saveVerifiedOffset(android.content.Context context,String profile,int value,java.util.function.BooleanSupplier verified) {
        if(profile==null||profile.isEmpty()||value< -20||value>20||verified==null||!verified.getAsBoolean())return false;
        AppPreferences.setSoundMeterCalibrationOffset(context,profile,value);return true;
    }
}
