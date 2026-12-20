package app.inairos.toolkit;

enum WifiQrSecurity {
    WPA("WPA/WPA2-Personal", "WPA"),
    OPEN("None · Open network", "nopass"),
    WEP("WEP · Legacy", "WEP"),
    OWE("Enhanced Open", "OWE"),
    SAE("WPA3-Personal", "SAE"),
    EAP("WPA/WPA2-Enterprise", "WPA2-EAP"),
    ENTERPRISE_MANUAL("WPA3-Enterprise · Manual setup", "enterprise-manual"),
    ENTERPRISE_192_MANUAL("WPA3-Enterprise 192-bit · Manual setup", "enterprise-192-manual"),
    ENTERPRISE_LINK("WPA3-Enterprise · Setup link only", "enterprise-setup-link"),
    ENTERPRISE_192_LINK("WPA3-Enterprise 192-bit · Setup link only", "enterprise-192-setup-link");
    final String label, token;
    WifiQrSecurity(String label, String token) { this.label = label; this.token = token; }
    boolean setupLink(){return this==ENTERPRISE_LINK||this==ENTERPRISE_192_LINK;}
    boolean manualSetup(){return this==ENTERPRISE_MANUAL||this==ENTERPRISE_192_MANUAL;}
    boolean enterprise192(){return this==ENTERPRISE_192_MANUAL||this==ENTERPRISE_192_LINK;}
    boolean passwordRequired() { return this != OPEN && this != OWE && !setupLink() && !manualSetup(); }
    static boolean validSetupUrl(String value){
        try{java.net.URI uri=new java.net.URI(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost()!=null
                && !uri.getHost().isBlank() && uri.getRawUserInfo()==null;
        }catch(Exception ignored){return false;}
    }
    static org.json.JSONObject options(String value) {
        try { return new org.json.JSONObject(value); }
        catch (Exception ignored) { return new org.json.JSONObject(); }
    }
    static WifiQrSecurity fromStored(String value) {
        if (value == null || value.isBlank()) return WPA;
        if(value.trim().startsWith("{")) value=options(value).optString("security","invalid");
        for (WifiQrSecurity item : values()) if (item.token.equalsIgnoreCase(value.trim())) return item;
        if ("WPA2".equalsIgnoreCase(value.trim())) return WPA;
        return null;
    }
}
