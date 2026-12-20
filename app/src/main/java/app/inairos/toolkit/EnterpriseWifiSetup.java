package app.inairos.toolkit;

import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Human-readable setup notes, never a provisioning profile or a credential container. */
final class EnterpriseWifiSetup {
    private EnterpriseWifiSetup() {}

    static String eapMethod(WifiQrSecurity mode, JSONObject options) {
        return options.optString("eap", mode!=null && mode.enterprise192()?"TLS":"PEAP");
    }

    static String phase2(WifiQrSecurity mode, JSONObject options) {
        String method=eapMethod(mode,options);
        return options.optString("phase", method.equals("PEAP")||method.equals("TTLS")?"MSCHAPV2":"");
    }

    static String validationError(String ssid, WifiQrSecurity mode, JSONObject options) {
        if(mode==null || !mode.manualSetup())return "Select a supported manual enterprise setup mode";
        if(ssid==null || ssid.isBlank())return "Enter the network name (SSID)";
        if(ssid.getBytes(StandardCharsets.UTF_8).length>32)return "SSID must be 32 UTF-8 bytes or fewer";
        if(!safeLine(ssid))return "SSID cannot contain line breaks, control or invisible formatting characters";
        if(options==null)return "Enter valid enterprise setup details";
        String[] keys={"eap","phase","identity","anonymous","domain"};
        for(String key:keys) {
            if(options.has(key) && !(options.opt(key) instanceof String))return "Enterprise setup fields must be text";
            if(!safeLine(options.optString(key)))return "Enterprise setup fields cannot contain line breaks, control or invisible formatting characters";
        }
        if(options.has("hidden") && !(options.opt("hidden") instanceof Boolean))return "Select a valid hidden network setting";
        String method=eapMethod(mode,options),phase=phase2(mode,options);
        if(mode.enterprise192() && !method.equals("TLS"))return "WPA3-Enterprise 192-bit requires EAP-TLS";
        boolean valid=switch(method) {
            case "PEAP" -> phase.equals("MSCHAPV2")||phase.equals("GTC");
            case "TTLS" -> phase.equals("MSCHAPV2")||phase.equals("PAP")||phase.equals("GTC");
            case "PWD","TLS" -> phase.isEmpty();
            default -> false;
        };
        return valid?"":"Select a supported EAP method and matching Phase 2 authentication";
    }

    static String payload(String ssid, WifiQrSecurity mode, JSONObject options) {
        if(!validationError(ssid,mode,options).isEmpty())return "";
        String method=eapMethod(mode,options),phase=phase2(mode,options);
        StringBuilder text=new StringBuilder("Wi-Fi manual setup\nSSID: ").append(ssid)
                .append("\nSecurity: WPA3-Enterprise").append(mode.enterprise192()?" 192-bit":"")
                .append("\nEAP: ").append(method);
        if(!phase.isEmpty())text.append("\nPhase 2: ").append(phase);
        appendOptional(text,"Identity",options.optString("identity"));
        appendOptional(text,"Anonymous identity",options.optString("anonymous"));
        appendOptional(text,"Server domain",options.optString("domain"));
        text.append("\nHidden: ").append(options.optBoolean("hidden",false)?"yes":"no")
                .append("\nOn scanning device: open Wi-Fi settings; add this network.");
        if(!method.equals("PWD"))text.append("\nSelect/trust admin-provided CA; verify server domain. Never bypass validation.");
        if(method.equals("TLS"))text.append("\nSelect client certificate + private key on scanning device.");
        else text.append("\nGet credentials separately from admin; enter on scanning device.");
        if(mode.enterprise192())text.append("\nRequires 192-bit-compatible credentials and device.");
        return text.toString();
    }

    private static void appendOptional(StringBuilder text,String label,String value) {
        if(!value.isEmpty())text.append('\n').append(label).append(": ").append(value);
    }

    private static boolean safeLine(String value) {
        for(int offset=0;offset<value.length();) {
            int codePoint=value.codePointAt(offset),type=Character.getType(codePoint);
            if(Character.isISOControl(codePoint) || type==Character.LINE_SEPARATOR
                    || type==Character.PARAGRAPH_SEPARATOR || type==Character.FORMAT
                    || type==Character.SURROGATE)return false;
            offset+=Character.charCount(codePoint);
        }
        return true;
    }
}
