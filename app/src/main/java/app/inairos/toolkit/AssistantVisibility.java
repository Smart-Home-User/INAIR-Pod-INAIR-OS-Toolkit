package app.inairos.toolkit;

/** Conservative visibility evidence; a voice session's mShown flag alone is stale on INAIR. */
final class AssistantVisibility {
    static boolean isVisible(String session, String windows, boolean external) {
        String owner = null;
        boolean shown = false;
        for (String line : session.split("\n")) {
            line = line.trim();
            if (line.startsWith("mComponent=") && line.contains("/"))
                owner = line.substring("mComponent=".length(), line.indexOf('/'));
            if (line.equals("mShown=true")) shown = true;
        }
        if (!shown || owner == null || owner.isEmpty()) return false;
        for (String block : windows.split("(?m)^\\s*Window #\\d+ ")) {
            String header = block.split("\n", 2)[0];
            if (!header.contains(owner + "/")) continue;
            // Do not mistake the selected provider's ordinary search/home activity for its assistant.
            String lower = header.toLowerCase(java.util.Locale.ROOT);
            if (!lower.contains("assistant") && !block.contains("ty=VOICE_INTERACTION")) continue;
            if (!block.contains("mHasSurface=true") || !block.contains("isReadyForDisplay()=true")
                    || !block.matches("(?s).*\\bisVisible=true\\b.*")) continue;
            if (!external && !block.matches("(?s).*\\bmDisplayId=0\\b.*")) continue;
            return true;
        }
        return false;
    }
}
