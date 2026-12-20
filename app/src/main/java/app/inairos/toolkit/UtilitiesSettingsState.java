package app.inairos.toolkit;
/** Public UI values only; no audio buffers or private settings. */
record UtilitiesSettingsState(int selected,String status,String detail,String reading,String quality,
        boolean serviceAvailable,boolean live,boolean soundRequested,boolean microphonePermission,
        boolean canCalibrateSound,boolean levelRelative,boolean levelCalibrating,
        boolean magneticBaseline,boolean compassGuide,String soundWeighting,
        boolean trueNorth,String northOffset,boolean locating,String soundResponse,
        String magnetAlert,String magnetResponse,String soundTrebleBoost) {
    // soundTrebleBoost is "Auto" / "Off" (the Sound Meter's high-pitch correction), shown on its own button.
    UtilitiesSettingsState(int selected,String status,String detail,String reading,String quality,
            boolean serviceAvailable,boolean live,boolean soundRequested,boolean microphonePermission,
            boolean canCalibrateSound,boolean levelRelative,boolean levelCalibrating,
            boolean magneticBaseline,boolean compassGuide,String soundWeighting,
            boolean trueNorth,String northOffset,boolean locating,String soundResponse,
            String magnetAlert,String magnetResponse){
        this(selected,status,detail,reading,quality,serviceAvailable,live,soundRequested,microphonePermission,
                canCalibrateSound,levelRelative,levelCalibrating,magneticBaseline,compassGuide,soundWeighting,
                trueNorth,northOffset,locating,soundResponse,magnetAlert,magnetResponse,"");
    }
    // soundWeighting is the Sound Meter's weighting unit ("dB(A)"), shown on its button.
    // soundResponse is "Slow" / "Fast" (time weighting), shown on its own button.
    // magnetAlert ("±20 µT" / "Off") and magnetResponse ("Slow" / "Fast"): the Magnetometer settings.
    UtilitiesSettingsState(int selected,String status,String detail,String reading,String quality,
            boolean serviceAvailable,boolean live,boolean soundRequested,boolean microphonePermission,
            boolean canCalibrateSound,boolean levelRelative,boolean levelCalibrating,
            boolean magneticBaseline,boolean compassGuide,String soundWeighting,
            boolean trueNorth,String northOffset,boolean locating,String soundResponse){
        this(selected,status,detail,reading,quality,serviceAvailable,live,soundRequested,microphonePermission,
                canCalibrateSound,levelRelative,levelCalibrating,magneticBaseline,compassGuide,soundWeighting,
                trueNorth,northOffset,locating,soundResponse,"","");
    }
    UtilitiesSettingsState(int selected,String status,String detail,String reading,String quality,
            boolean serviceAvailable,boolean live,boolean soundRequested,boolean microphonePermission,
            boolean canCalibrateSound,boolean levelRelative,boolean levelCalibrating,
            boolean magneticBaseline,boolean compassGuide,String soundWeighting,
            boolean trueNorth,String northOffset,boolean locating){
        this(selected,status,detail,reading,quality,serviceAvailable,live,soundRequested,microphonePermission,
                canCalibrateSound,levelRelative,levelCalibrating,magneticBaseline,compassGuide,soundWeighting,
                trueNorth,northOffset,locating,"");
    }
    UtilitiesSettingsState(int selected,String status,String detail,String reading,String quality,
            boolean serviceAvailable,boolean live,boolean soundRequested,boolean microphonePermission,
            boolean canCalibrateSound,boolean levelRelative,boolean levelCalibrating,
            boolean magneticBaseline,boolean compassGuide){
        this(selected,status,detail,reading,quality,serviceAvailable,live,soundRequested,microphonePermission,
                canCalibrateSound,levelRelative,levelCalibrating,magneticBaseline,compassGuide,"");
    }
    UtilitiesSettingsState(int selected,String status,String detail,String reading,String quality,
            boolean serviceAvailable,boolean live,boolean soundRequested,boolean microphonePermission,
            boolean canCalibrateSound,boolean levelRelative,boolean levelCalibrating,
            boolean magneticBaseline,boolean compassGuide,String soundWeighting){
        this(selected,status,detail,reading,quality,serviceAvailable,live,soundRequested,microphonePermission,
                canCalibrateSound,levelRelative,levelCalibrating,magneticBaseline,compassGuide,soundWeighting,
                false,"",false);
    }
}
