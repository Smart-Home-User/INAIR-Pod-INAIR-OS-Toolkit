package app.inairos.toolkit;

/** Type 0A on the UE130D. A USB completion is not necessarily one whole picture. */
final class DepstechFrames {
    private static final byte[] PREFIX = {(byte) 0xaa, (byte) 0xbb, 10, (byte) 0xfb, 1};
    private static final int HEADER = 12;
    private static final int START = 0, SOI = 1, MARKER = 2, CODE = 3, HIGH = 4, LOW = 5,
            SEGMENT = 6, ENTROPY = 7, ESCAPE = 8;
    private final byte[] image = new byte[2 * 1024 * 1024];
    private final byte[] possibleHeader = new byte[PREFIX.length];
    private int buffered;
    private int header, id, last = -1, used, state, marker, remaining;
    private boolean scan;
    int headers, starts, complete;
    private static final int BLOCK = 512;
    private String issue;
    private boolean longTransfer;

    // A fixed summary for the existing Recent tests card. Never retain USB data in history.
    String incompleteStage() {
        if (issue != null) return issue;
        return longTransfer ? "Video - no block header" : "Video started";
    }

    private static boolean videoTag(byte[] data, int i) {
        return data[i] == PREFIX[0] && data[i + 1] == PREFIX[1] && data[i + 2] == PREFIX[2];
    }

    // Only select packet framing when a second type 0A tag is present at the
    // USB packet boundary. Validate each block before feeding its payload into
    // the same bounded JPEG reader. No searching for signatures inside images.
    private void blocks(byte[] data, int count, SupercameraPackets.Sink sink) {
        discard();
        int frame = data[5] & 255;
        int flag = data[6] & 255;
        for (int pos = 0; pos < count; pos += BLOCK) {
            int bytes = Math.min(BLOCK, count - pos);
            if (bytes <= HEADER || !videoTag(data, pos)) {
                reject("Video - missing block");
                return;
            }
            int length = (data[pos + 3] & 255) | ((data[pos + 4] & 255) << 8);
            // A short final packet may carry the full capacity or its actual size.
            if (length != BLOCK - 5 && length != bytes - 5) {
                reject("Video - block length");
                return;
            }
            if ((data[pos + 5] & 255) != frame) {
                reject("Video - block ID");
                return;
            }
            if ((data[pos + 6] & 255) != flag || data[pos + 7] != 0 || flag > 1) {
                reject("Video - block flags");
                return;
            }
            int start = pos == 0 ? 0 : pos + HEADER;
            // Thumbnail markers inside a length-delimited segment are ordinary payload.
            if (pos > 0 && bytes >= HEADER + 2 && data[start] == -1 && data[start + 1] == -40
                    && !(state == SEGMENT && remaining >= 2)) {
                reject("Video - new picture");
                return;
            }
            int before = complete;
            if (!consume(data, start, pos + bytes, sink)) {
                if (complete == before) reject("Video - JPEG rejected");
                return;
            }
            if (header != HEADER) break;
        }
        if (header == HEADER) reject("Video - no JPEG end");
        // Never splice a packetized picture onto a later USB completion.
        discard();
    }

    private void reject(String reason) {
        if (issue == null) issue = reason; // Show the first packet error for this trial.
        discard();
    }

    void accept(byte[] data, int count, SupercameraPackets.Sink sink) {
        if (count <= 0 || count > data.length) { discard(); return; }
        if (count > BLOCK && videoTag(data, 0)) longTransfer = true;
        if (count >= BLOCK + 3 && videoTag(data, 0) && data[3] == PREFIX[3] && data[4] == PREFIX[4]
                && videoTag(data, BLOCK)) {
            blocks(data, count, sink);
            return;
        }
        // A fresh envelope supersedes any unfinished image. A repeated counter without
        // SOI has no proven continuation semantics. Never join two envelopes by guesswork.
        int offset = 0;
        if (header == HEADER && (buffered != 0 || data[0] == PREFIX[0])) {
            // AA alone is also ordinary compressed data. Delay the decision if the prefix
            // straddles a transfer boundary, then replay a false prefix into the JPEG.
            while (offset < count && buffered < PREFIX.length && data[offset] == PREFIX[buffered])
                possibleHeader[buffered++] = data[offset++];
            if (buffered == PREFIX.length) {
                discard();
                header = PREFIX.length;
            } else if (offset == count) {
                return;
            } else {
                int replay = buffered;
                buffered = 0;
                if (!consume(possibleHeader, 0, replay, sink)) return;
            }
        }
        consume(data, offset, count, sink);
    }

    private boolean consume(byte[] data, int offset, int endExclusive, SupercameraPackets.Sink sink) {
        for (int i = offset; i < endExclusive; i++) {
            int x = data[i] & 255;
            if (header < HEADER) {
                if ((header < PREFIX.length && data[i] != PREFIX[header])
                        || (header == 6 && x > 1) || (header == 7 && x != 0)) {
                    discard();
                    return false;
                }
                if (header == 5) id = x;
                if (++header == HEADER) headers++;
                continue;
            }
            if (used == image.length) { discard(); return false; }
            image[used++] = data[i];
            // Skip length-delimited JPEG segments, including any embedded thumbnail.
            // Only an unescaped EOI after SOS finishes the outer image.
            switch (state) {
                case START -> {
                    if (x != 255) { discard(); return false; }
                    state = SOI;
                }
                case SOI -> {
                    if (x != 216) { discard(); return false; }
                    starts++;
                    state = MARKER;
                }
                case MARKER -> {
                    if (x != 255) { discard(); return false; }
                    state = CODE;
                }
                case ENTROPY -> { if (x == 255) state = ESCAPE; }
                case CODE, ESCAPE -> {
                    if (x == 255) continue;
                    if (state == ESCAPE && (x == 0 || (x >= 208 && x <= 215))) {
                        state = ENTROPY;
                    } else if (x == 217 && scan) {
                        if (id != last) {
                            last = id;
                            complete++;
                            sink.frame(image, used);
                        }
                        discard();
                    } else if (x < 192 || (x >= 208 && x <= 217)) {
                        discard();
                        return false;
                    } else {
                        marker = x;
                        state = HIGH;
                    }
                }
                case HIGH -> { remaining = x << 8; state = LOW; }
                case LOW -> {
                    remaining += x;
                    if (remaining < 2) { discard(); return false; }
                    remaining -= 2;
                    if (remaining == 0) endSegment();
                    else state = SEGMENT;
                }
                case SEGMENT -> { if (--remaining == 0) endSegment(); }
                default -> throw new IllegalStateException();
            }
        }
        return true;
    }

    private void endSegment() {
        if (marker == 218) scan = true;
        state = marker == 218 ? ENTROPY : MARKER;
    }

    void discard() {
        buffered = header = used = 0;
        state = START;
        scan = false;
    }
}
