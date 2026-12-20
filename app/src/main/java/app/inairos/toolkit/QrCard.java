package app.inairos.toolkit;

import android.content.Context;
import android.net.Uri;

final class QrCard {
    private QrCard() {}

    static boolean savedContainsWifiPassword(Context context) {
        if (!AppPreferences.hasQrCard(context) || AppPreferences.getQrType(context) != AppPreferences.QrType.WIFI) return false;
        WifiQrSecurity security = WifiQrSecurity.fromStored(AppPreferences.getQrExtra(context));
        return security == null || security.passwordRequired();
    }

    static String payload(Context context) {
        synchronized (AppPreferences.class) {
        if (!AppPreferences.hasQrCard(context)) return "";
        AppPreferences.QrType type = AppPreferences.getQrType(context);
        String primary = AppPreferences.getQrPrimary(context);
        String secondary = AppPreferences.getQrSecondary(context);
        String extra = AppPreferences.getQrExtra(context).trim();
        return payload(type, primary, secondary, extra);
        }
    }

    static String payload(AppPreferences.QrType type, String primary, String secondary, String extra) {
        if (type != AppPreferences.QrType.WIFI) { primary = primary.trim(); secondary = secondary.trim(); }
        return switch (type) {
            case WEBSITE, TEXT -> primary;
            case WIFI -> wifiPayload(primary, secondary, extra);
            case CONTACT -> "MECARD:N:" + mecardEscape(primary)
                    + ";TEL:" + mecardEscape(secondary)
                    + ";EMAIL:" + mecardEscape(extra) + ";;";
            case EMAIL -> "mailto:" + Uri.encode(primary, "@._-+")
                    + (secondary.isBlank() ? "" : "?subject=" + Uri.encode(secondary))
                    + (extra.isBlank() ? "" : (secondary.isBlank() ? "?" : "&")
                    + "body=" + Uri.encode(extra));
            case PHONE -> secondary.isBlank() ? "tel:" + primary
                    : "smsto:" + primary + ":" + secondary;
            case LOCATION -> "geo:" + primary + "," + secondary
                    + (extra.isBlank() ? "" : "?q=" + Uri.encode(
                    primary + "," + secondary + "(" + extra + ")"));
        };
    }

    private static String wifiPayload(String ssid, String password, String security) {
        WifiQrSecurity value = WifiQrSecurity.fromStored(security);
        if (value == null || (value.passwordRequired() && password.isEmpty())) return ""; // Never silently reinterpret unsupported saved security.
        if(value.setupLink())return WifiQrSecurity.validSetupUrl(ssid.trim())?ssid.trim():"";
        org.json.JSONObject options=WifiQrSecurity.options(security);
        if(value.manualSetup())return EnterpriseWifiSetup.payload(ssid,value,options);
        String enterprise="";
        if(value==WifiQrSecurity.EAP) {
            String method=options.optString("eap"),phase=options.optString("phase"),identity=options.optString("identity");
            if(identity.isBlank() || !(method.equals("PEAP")||method.equals("TTLS")||method.equals("PWD"))) return "";
            if(!method.equals("PWD") && !(phase.equals("MSCHAPV2")||phase.equals("PAP")||phase.equals("GTC"))) return "";
            if(method.equals("PEAP") && phase.equals("PAP")) return "";
            enterprise=";E:"+method+";I:"+wifiEscape(identity);
            if(!options.optString("anonymous").isEmpty()) enterprise+=";A:"+wifiEscape(options.optString("anonymous"));
            if(!method.equals("PWD")) enterprise+=";PH2:"+phase;
        }
        return "WIFI:T:" + (value==WifiQrSecurity.OWE?"nopass":value.token) + ";S:" + wifiEscape(ssid)
                + (value.passwordRequired() ? ";P:" + wifiEscape(password) : "") + enterprise
                + (options.optBoolean("hidden",false)?";H:true":"") + ";;";
    }

    static String displayTarget(Context context) {
        if (!AppPreferences.hasQrCard(context)) return "";
        AppPreferences.QrType type = AppPreferences.getQrType(context);
        String value = AppPreferences.getQrPrimary(context);
        if (type != AppPreferences.QrType.WIFI) value = value.trim();
        WifiQrSecurity security=WifiQrSecurity.fromStored(AppPreferences.getQrExtra(context));
        if (type == AppPreferences.QrType.WEBSITE || (type==AppPreferences.QrType.WIFI&&security!=null&&security.setupLink())) {
            try {
                String host = Uri.parse(value).getHost();
                return host == null ? value : host;
            } catch (RuntimeException ignored) { return value; }
        }
        return switch (type) {
            case WIFI -> security!=null&&security.manualSetup()?"Manual setup · "+value:value;
            case CONTACT -> "Contact · " + value;
            case EMAIL -> value;
            case PHONE -> value;
            case LOCATION -> "Map location";
            case TEXT -> "Text card";
            default -> value;
        };
    }

    static String defaultLabel(AppPreferences.QrType type, WifiQrSecurity security) {
        if(type==AppPreferences.QrType.WIFI && security!=null) {
            if(security.manualSetup())return "Scan for manual Wi-Fi setup";
            if(security.setupLink())return "Scan to open Wi-Fi setup website";
        }
        return defaultLabel(type);
    }

    static String defaultLabel(AppPreferences.QrType type) {
        return switch (type) {
            case WEBSITE -> "Scan to open this website";
            case WIFI -> "Scan to join this Wi-Fi network";
            case TEXT -> "Scan to view this message";
            case CONTACT -> "Scan to save this contact";
            case EMAIL -> "Scan to send an email";
            case PHONE -> "Scan to call or send a message";
            case LOCATION -> "Scan to open this location";
        };
    }

    private static String wifiEscape(String value) {
        return value.replace("\\", "\\\\").replace(";", "\\;")
                .replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"");
    }

    private static String mecardEscape(String value) {
        return value.replace("\\", "\\\\").replace(";", "\\;")
                .replace(":", "\\:");
    }
}
