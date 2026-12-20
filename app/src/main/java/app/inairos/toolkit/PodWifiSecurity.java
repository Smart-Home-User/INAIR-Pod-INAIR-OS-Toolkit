package app.inairos.toolkit;

import java.nio.charset.StandardCharsets;

/** Input rules only; credentials are never persisted or included in diagnostics. */
final class PodWifiSecurity {
    static final int OPEN=0, PSK=1, SAE=2, OWE=3, ENTERPRISE=4, UNSUPPORTED=5;
    private PodWifiSecurity() {}
    static int fromCapabilities(String value) {
        String c=value==null ? "" : value.toUpperCase(java.util.Locale.ROOT);
        if(c.contains("EAP") || c.contains("SUITE_B")) return ENTERPRISE;
        if(c.contains("WAPI") || c.contains("WEP")) return UNSUPPORTED;
        // A transition network can be joined using WPA2 without downgrading SAE-only networks.
        if(c.contains("PSK")) return PSK;
        if(c.contains("SAE")) return SAE;
        if(c.contains("OWE")) return OWE;
        if(c.contains("RSN") || c.contains("WPA") || c.contains("DPP")) return UNSUPPORTED;
        return OPEN;
    }
    static String label(int type) {
        return switch(type) {
            case PSK -> "WPA/WPA2"; case SAE -> "WPA3"; case OWE -> "Enhanced open";
            case ENTERPRISE -> "Enterprise"; case UNSUPPORTED -> "Advanced security";
            default -> "Open";
        };
    }
    static String passwordError(int type,String value) {
        String p=value==null ? "" : value;
        if(type==PSK) {
            if(p.matches("[0-9a-fA-F]{64}")) return "";
            if(p.length()<8 || p.length()>63) return "Use 8–63 characters";
            for(int i=0;i<p.length();i++) if(p.charAt(i)<32 || p.charAt(i)>126)
                return "Use standard keyboard characters";
        } else if(type==SAE) {
            int bytes=p.getBytes(StandardCharsets.UTF_8).length;
            if(bytes<1 || bytes>63) return "Use 1–63 bytes";
            for(int i=0;i<p.length();i++) if(Character.isISOControl(p.charAt(i)))
                return "Password contains a control character";
        } else if(type!=OPEN && type!=OWE) return "Use Android settings for this network";
        return "";
    }
    static String quote(String value) {
        return "\""+value.replace("\\","\\\\").replace("\"","\\\"")+"\"";
    }
    static String unquote(String value) {
        if(value==null || "<unknown ssid>".equals(value)) return "";
        if(value.length()>1 && value.charAt(0)=='\"' && value.endsWith("\""))
            return value.substring(1,value.length()-1);
        return value;
    }
}
